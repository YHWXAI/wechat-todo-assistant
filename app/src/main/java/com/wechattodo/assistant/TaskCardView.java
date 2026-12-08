package com.wechattodo.assistant;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.ZoneId;
import java.util.function.Consumer;
import java.util.regex.Pattern;

final class TaskCardView extends FrameLayout {
    enum Mode { COLLAPSED, EXPANDED }

    private static final int INK = SoftSurface.INK;
    private static final int MUTED = 0xff69736e;
    private static final int OVERDUE = ThemeUi.RED;
    private static final int ACTIVE = ThemeUi.GREEN;
    private static final Pattern COUNTDOWN_NUMBERS = Pattern.compile("[0-9]+");
    private final TaskStore.Task task;
    private final LinearLayout content;
    private final LinearLayout swipeActions;
    private final int swipeWidth;
    private final int touchSlop;
    private final Consumer<TaskCardView> onSwipeStarted;
    private final FrameLayout iconTile;
    private final TextView preview;
    private final TextView body;
    private android.view.View photos;
    private final TextView deadline;
    private final TextView countdown;
    private final LinearLayout schedule;
    private final TextView fullDeadline;
    private final TextView expandedCountdown;
    private final LinearLayout actions;
    private Mode mode;
    private boolean clockOnly;
    private final TextView sender;
    private boolean swipeOpen;
    private boolean trackingSwipe;
    private boolean swiping;
    private float downX;
    private float downY;
    private float initialOffset;

    TaskCardView(Context context, TaskStore.Task task, TaskCardSource source, Drawable applicationIcon,
                 Mode mode, Runnable delete, Runnable postpone, Runnable complete,
                 Consumer<TaskCardView> onSwipeStarted) {
        super(context);
        this.task = task;
        this.onSwipeStarted = onSwipeStarted;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        swipeWidth = dp(180);
        int color = SoftSurface.BG;
        setElevation(0);
        setOutlineSpotShadowColor(0xff84948b);
        setBackground(rounded(color, 0));
        setClipToOutline(true);
        setFocusable(true);

        swipeActions = new LinearLayout(context);
        swipeActions.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        addSwipeAction(R.string.task_card_complete, complete, 0xff448cca, !task.done());
        addSwipeAction(R.string.task_card_postpone, postpone, 0xffd99530, !task.done());
        addSwipeAction(R.string.task_card_delete, delete, 0xffe56661, true);
        swipeActions.setVisibility(INVISIBLE);
        swipeActions.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        addView(swipeActions, new FrameLayout.LayoutParams(swipeWidth, LayoutParams.MATCH_PARENT, getLayoutDirection()==LAYOUT_DIRECTION_RTL ? Gravity.START : Gravity.END));

        content = column();
        content.setDuplicateParentStateEnabled(true);
        content.setBackground(new RippleDrawable(ColorStateList.valueOf(0x24225138), new ColorDrawable(color), null));
        addView(content, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        content.addView(header, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        iconTile = new FrameLayout(context);
        header.setClipChildren(false);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        iconTile.setBackground(new SoftSurface(iconTile,11,false));
        iconTile.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (applicationIcon != null || source.app() == null) {
            ImageView icon = new ImageView(context);
            if (applicationIcon != null) {
                icon.setImageDrawable(applicationIcon);
            } else {
                icon.setImageResource(TaskStore.CLIPBOARD_SOURCE.equals(task.source()) ? R.mipmap.ic_launcher : R.drawable.manual_source);
            }
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            FrameLayout.LayoutParams iconParams = new FrameLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER);
            iconParams.setMargins(dp(5), dp(5), dp(5), dp(5));
            iconTile.addView(icon, iconParams);
        } else {
            String abbreviation = source.app().label.substring(0, 1);
            TextView fallback = text(abbreviation, 16, ACTIVE, true);
            fallback.setGravity(Gravity.CENTER);
            iconTile.addView(fallback, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }
        header.addView(iconTile, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout copy = column();
        LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
        copyParams.setMarginStart(dp(10));
        copyParams.setMarginEnd(dp(8));
        header.addView(copy, copyParams);
        sender = text(source.title()+PhotoStore.badge(context,"t"+task.id()), 12, MUTED, false);
        sender.setSingleLine(true);
        sender.setEllipsize(TextUtils.TruncateAt.END);
        sender.setTextAlignment(TEXT_ALIGNMENT_VIEW_START);
        preview = text(task.display(), 16, INK, true);
        preview.setMaxLines(2);
        preview.setEllipsize(TextUtils.TruncateAt.END);
        preview.setTextAlignment(TEXT_ALIGNMENT_VIEW_START);
        copy.addView(preview);
        copy.addView(sender);

        LinearLayout times = column();
        times.setGravity(Gravity.END);
        header.addView(times, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        deadline = text("", 12, INK, true);
        deadline.setGravity(Gravity.END);
        deadline.setMaxLines(1);
        deadline.setEllipsize(TextUtils.TruncateAt.END);
        deadline.setMaxWidth(dp(128));
        times.addView(deadline, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        countdown = text("", 12, MUTED, false);
        countdown.setGravity(Gravity.END);
        countdown.setMaxLines(1);
        countdown.setEllipsize(TextUtils.TruncateAt.END);
        countdown.setMaxWidth(dp(128));
        addBelow(times, countdown, 2);
        CharSequence expandedText=task.body();
        if(task.title()!=null&&!task.title().isBlank()&&!task.body().equals(task.title())){
            android.text.SpannableString full=new android.text.SpannableString(task.title()+"\n"+task.body());
            full.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),0,task.title().length(),0);
            expandedText=full;
        }
        body = text(task.body(), 17, INK, false);
        body.setText(expandedText);
        if (task.done()) {
            preview.setPaintFlags(preview.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            body.setPaintFlags(body.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        }
        addBelow(content, body, 10);

        schedule = new LinearLayout(context);
        schedule.setGravity(Gravity.CENTER_VERTICAL);
        fullDeadline = text("", 14, MUTED, false);
        LinearLayout.LayoutParams deadlineParams = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
        deadlineParams.setMarginEnd(dp(8));
        schedule.addView(fullDeadline, deadlineParams);
        expandedCountdown = text("", 13, MUTED, false);
        expandedCountdown.setGravity(Gravity.END);
        expandedCountdown.setMaxWidth(dp(148));
        schedule.addView(expandedCountdown, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scheduleParams = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        scheduleParams.topMargin = dp(12);
        content.addView(schedule, scheduleParams);

        actions = new LinearLayout(context);
        actions.setClipChildren(false);
        addCardAction(R.string.task_card_delete, delete, OVERDUE, true, 0);
        addCardAction(R.string.task_card_postpone, postpone, ACTIVE, !task.done(), 8);
        addCardAction(R.string.task_card_complete, complete, ACTIVE, !task.done(), 8);
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        actionParams.topMargin = dp(8);
        content.addView(actions, actionParams);
        setMode(mode);
    }

    void setMode(Mode mode) {
        if (this.mode == mode) return;
        this.mode = mode;
        boolean expanded = mode == Mode.EXPANDED;
        int horizontal = dp(expanded ? 18 : 15);
        int vertical = dp(expanded ? 16 : 13);
        content.setPadding(horizontal, vertical, horizontal, vertical);
        content.setMinimumHeight(dp(expanded ? 152 : 75));
        setSelected(expanded);
        content.setGravity(expanded ? Gravity.TOP : Gravity.CENTER_VERTICAL);
        var iconParams = iconTile.getLayoutParams();
        iconParams.width = iconParams.height = dp(expanded ? 40 : 32);
        sender.setTextSize(expanded?16:12);
        sender.setTypeface(expanded?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
        sender.setTextColor(expanded?INK:MUTED);
        sender.setPadding(0,expanded?0:dp(4),0,0);
        iconTile.setLayoutParams(iconParams);
        preview.setVisibility(expanded ? GONE : VISIBLE);
        body.setVisibility(expanded ? VISIBLE : GONE);
        if(expanded&&!PhotoStore.ids(getContext(),"t"+task.id()).isEmpty()){
            photos=new Photos().strip((android.app.Activity)getContext(),"t"+task.id(),null);
            content.addView(photos,content.indexOfChild(body)+1,new LinearLayout.LayoutParams(-1,-2));
        }else if(photos!=null){content.removeView(photos);photos=null;}
        deadline.setVisibility(expanded ? GONE : VISIBLE);
        countdown.setVisibility(expanded ? GONE : VISIBLE);
        schedule.setVisibility(expanded ? VISIBLE : GONE);
        actions.setVisibility(expanded ? VISIBLE : GONE);
        refreshTime(System.currentTimeMillis());
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int type = event.getActionMasked();
        if (type == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            downY = event.getY();
            initialOffset = content.getTranslationX();
            // Horizontal gestures inside the attachment strip scroll images, not task actions.
            trackingSwipe = photos==null || downY<content.getTop()+photos.getTop()
                    || downY>content.getTop()+photos.getBottom();
        } else if (type == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1) {
            float dx = event.getX() - downX;
            float dy = Math.abs(event.getY() - downY);
            if (trackingSwipe && Math.max(Math.abs(dx), dy) > touchSlop) {
                trackingSwipe = false;
                if (Math.abs(dx) > dy) {
                    swiping = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    onSwipeStarted.accept(this);
                    content.animate().cancel();
                    swipeActions.setVisibility(VISIBLE);
                }
            }
            if (swiping) content.setTranslationX(Math.max(-swipeWidth, Math.min(0, initialOffset + dx)));
        } else if (type == MotionEvent.ACTION_POINTER_DOWN) {
            trackingSwipe = false;
        }

        boolean handled = super.dispatchTouchEvent(event);
        if (type == MotionEvent.ACTION_UP || type == MotionEvent.ACTION_CANCEL) {
            trackingSwipe = false;
            if (swiping) {
                swiping = false;
                float reveal = -content.getTranslationX();
                boolean open = type == MotionEvent.ACTION_CANCEL ? swipeOpen
                        : reveal >= swipeWidth * (swipeOpen ? 2f / 3 : 1f / 3);
                settleSwipe(open);
            }
        }
        return handled;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        return swiping || super.onInterceptTouchEvent(event);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!swiping) return super.onTouchEvent(event);
        cancelLongPress();
        setPressed(false);
        return true;
    }

    boolean closeSwipe() {
        if (!swipeOpen) return false;
        settleSwipe(false);
        return true;
    }

    private void settleSwipe(boolean open) {
        swipeOpen = open;
        swipeActions.setImportantForAccessibility(open
                ? IMPORTANT_FOR_ACCESSIBILITY_AUTO : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        float target = open ? -swipeWidth : 0;
        content.animate().cancel();
        if (content.getTranslationX() == target || !ValueAnimator.areAnimatorsEnabled()) {
            content.setTranslationX(target);
            swipeActions.setVisibility(open ? VISIBLE : INVISIBLE);
            return;
        }
        content.animate().translationX(target).setDuration(180).setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> swipeActions.setVisibility(swipeOpen ? VISIBLE : INVISIBLE)).start();
    }

    private void addSwipeAction(int label, Runnable listener, int color, boolean enabled) {
        Button button = action(label, () -> {
            if (closeSwipe()) listener.run();
        });
        button.setTextColor(0xFFFFFFFF);
        button.setTextSize(14);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(0, 0, 0, 0);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), new ColorDrawable(color), null));
        button.setEnabled(enabled);
        if (!enabled) button.setAlpha(0.55f);
        swipeActions.addView(button, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1));
    }

    TaskStore.Task task(){return task;}

    void setClockOnly(boolean value){
        clockOnly=value;
        deadline.setTextSize(value && task.due()!=null?18:13);
        refreshTime(System.currentTimeMillis());
    }

    long refreshTime(long now) {
        Long due = task.due();
        boolean expanded = mode == Mode.EXPANDED;
        String date = due == null ? "无截止时间" : expanded ? "截止 " + TaskTime.full(due, ZoneId.systemDefault())
                : clockOnly ? TaskGroups.clock(due,ZoneId.systemDefault()) : TaskTime.compact(due, now, ZoneId.systemDefault());
        String remaining = task.done() ? "已完成" : due == null ? "—" : TaskTime.remaining(due, now);
        TextView dateLabel = expanded ? fullDeadline : deadline;
        if (!TextUtils.equals(dateLabel.getText(), date)) dateLabel.setText(date);
        TextView remainingLabel = expanded ? expandedCountdown : countdown;
        if (!TextUtils.equals(remainingLabel.getText(), remaining)) {
            remainingLabel.setText(expanded ? emphasizeNumbers(remaining) : remaining);
        }
        int color = task.done() || due == null ? MUTED : due <= now ? OVERDUE : ACTIVE;
        deadline.setTextColor(color==OVERDUE?OVERDUE:INK);
        if(!expanded)countdown.setVisibility(due==null&&!task.done()?GONE:VISIBLE);
        if (remainingLabel.getCurrentTextColor() != color) remainingLabel.setTextColor(color);
        return task.done() || due == null ? Long.MAX_VALUE : TaskTime.nextChange(due, now);
    }

    private static CharSequence emphasizeNumbers(String remaining) {
        var numbers = COUNTDOWN_NUMBERS.matcher(remaining);
        if (!numbers.find()) return remaining;
        SpannableString text = new SpannableString(remaining);
        do {
            text.setSpan(new RelativeSizeSpan(1.8f), numbers.start(), numbers.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new StyleSpan(Typeface.BOLD), numbers.start(), numbers.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        } while (numbers.find());
        return text;
    }

    private void addCardAction(int label, Runnable listener, int color, boolean enabled, int spacing) {
        Button button = action(label, listener);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(0, 0, 0, 0);
        ThemeUi.button(button,label==R.string.task_card_complete);
        if(color==OVERDUE) button.setTextColor(color);
        button.setEnabled(enabled);
        if (!enabled) button.setAlpha(0.45f);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(48), 1);
        params.setMarginStart(dp(spacing));
        actions.addView(button, params);
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private Button action(int label, Runnable listener) {
        Button button = new Button(getContext(), null, android.R.attr.borderlessButtonStyle);
        button.setText(label);
        button.setTextColor(ACTIVE);
        button.setOnClickListener(view -> listener.run());
        return button;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(getContext());
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private void addBelow(LinearLayout parent, TextView view, int gap) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(gap);
        parent.addView(view, params);
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private int dp(int units) {
        return Math.round(units * getResources().getDisplayMetrics().density);
    }
}

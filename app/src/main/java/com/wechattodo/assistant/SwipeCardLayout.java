package com.wechattodo.assistant;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

class SwipeCardLayout extends FrameLayout {
    static final int ACTION_BLUE = 0xff386c98;
    static final int ACTION_AMBER = 0xff925f23;
    static final int ACTION_RED = 0xffb34640;

    private final LinearLayout swipeActions;
    private final int swipeWidth;
    private final int touchSlop;
    private Runnable onSwipeStarted = () -> {};
    private View content;
    private boolean swipeOpen;
    private boolean trackingSwipe;
    private boolean swiping;
    private float downX;
    private float downY;
    private float initialOffset;

    SwipeCardLayout(Context context) {
        super(context);
        swipeWidth = ThemeUi.dp(context, 180);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();

        swipeActions = new LinearLayout(context);
        swipeActions.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        swipeActions.setVisibility(INVISIBLE);
        swipeActions.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        addView(swipeActions, new LayoutParams(swipeWidth, LayoutParams.MATCH_PARENT,
                Gravity.RIGHT));
    }

    final void setSwipeContent(View view, Runnable onSwipeStarted) {
        content = view;
        this.onSwipeStarted = onSwipeStarted;
        addView(view, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int type = event.getActionMasked();
        if (type == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            downY = event.getY();
            initialOffset = content.getTranslationX();
            trackingSwipe = canStartSwipe(downY);
        } else if (type == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1) {
            float dx = event.getX() - downX;
            float dy = Math.abs(event.getY() - downY);
            if (trackingSwipe && Math.max(Math.abs(dx), dy) > touchSlop) {
                trackingSwipe = false;
                if (Math.abs(dx) > dy) {
                    swiping = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    onSwipeStarted.run();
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

    void showSwipeActions() {
        onSwipeStarted.run();
        swipeActions.setVisibility(VISIBLE);
        settleSwipe(true);
    }

    boolean canStartSwipe(float y) {
        return true;
    }

    final void addSwipeAction(CharSequence label, Runnable listener, int color, boolean enabled) {
        Button button = new Button(getContext(), null, android.R.attr.borderlessButtonStyle);
        button.setText(label);
        button.setOnClickListener(view -> {
            if (closeSwipe()) listener.run();
        });
        button.setTextColor(ThemeUi.buttonText(0xFFFFFFFF));
        button.setTextSize(14);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(0, 0, 0, 0);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22000000), new ColorDrawable(enabled ? color : ThemeUi.DISABLED_BG), null));
        button.setEnabled(enabled);
        swipeActions.addView(button, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1));
    }

}

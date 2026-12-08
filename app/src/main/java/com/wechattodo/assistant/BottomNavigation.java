package com.wechattodo.assistant;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.EnumMap;
import java.util.function.Consumer;

final class BottomNavigation extends FrameLayout {
    static final int BAR_COLOR = SoftSurface.BG;
    private static final int BAR_OFFSET = 12;
    private static final int ROW_HEIGHT = 68;
    private static final int ACTIVE = SoftSurface.INK;
    private static final int INACTIVE = 0xff606d66;

    enum Tab {
        HOME(R.string.nav_home, R.drawable.ic_nav_home), DAILY(R.string.nav_daily, R.drawable.ic_nav_daily),
        WORK(R.string.nav_work, R.drawable.ic_nav_work), SETTINGS(R.string.settings_title, R.drawable.ic_nav_settings),
        // Home shortcuts share the list frame without adding more bottom bar buttons.
        PARCEL(R.string.parcel_title,R.drawable.home_parcel), REPEAT(R.string.repeat_title,R.drawable.home_repeat),
        NOTES(R.string.notes,R.drawable.nav_notes), TIMER(R.string.timer,R.drawable.nav_timer);

        final int label;
        final int icon;

        Tab(int label, int icon) {
            this.label = label;
            this.icon = icon;
        }
    }

    private record TabItem(LinearLayout target, ImageView icon, TextView caption) {}

    private final EnumMap<Tab, TabItem> tabs = new EnumMap<>(Tab.class);

    BottomNavigation(Context context, Consumer<Tab> onTab, Runnable onAdd) {
        super(context);
        setClipChildren(false);
        View bar = new View(context);
        bar.setBackground(new SoftSurface(bar,28,false));
        FrameLayout.LayoutParams barParams = new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT,dp(ROW_HEIGHT));
        barParams.setMargins(dp(20),dp(BAR_OFFSET),dp(20),0);
        addView(bar,barParams);

        LinearLayout row = new LinearLayout(context);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        addTab(row, Tab.HOME, onTab);
        addTab(row, Tab.NOTES, onTab);
        row.addView(new View(context), slot());
        addTab(row, Tab.TIMER, onTab);
        addTab(row, Tab.SETTINGS, onTab);
        FrameLayout.LayoutParams rowParams = new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(ROW_HEIGHT));
        rowParams.setMargins(dp(30),dp(BAR_OFFSET),dp(30),0);
        addView(row, rowParams);

        add = new ImageButton(context);
        add.setContentDescription("新建");
        add.setImageResource(R.drawable.ic_nav_add);
        add.setImageTintList(ColorStateList.valueOf(SoftSurface.INK));
        add.setScaleType(ImageView.ScaleType.FIT_CENTER);
        add.setPadding(dp(12), dp(12), dp(12), dp(12));
        View well = new View(context);
        well.setBackground(new SoftSurface(well, 28, true));
        center(well, 56);
        GradientDrawable cap = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xfffafcf9, 0xffe0e6e1});
        cap.setShape(GradientDrawable.OVAL);
        cap.setStroke(dp(1), 0x88ffffff);
        add.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22556655),
                new android.graphics.drawable.InsetDrawable(cap, dp(5)), null));
        add.setOnClickListener(view -> onAdd.run());
        center(add, 56);
        select(Tab.HOME);
    }

    private ImageButton add;
    void enabled(boolean active){add.setEnabled(active);add.setAlpha(active?1f:.38f);}
    void longAdd(Runnable action){add.setOnLongClickListener(v->{action.run();return true;});}
    void choose(Consumer<Tab> pick){
        Context c=getContext();
        LinearLayout menu=new LinearLayout(c);menu.setOrientation(LinearLayout.VERTICAL);menu.setPadding(dp(14),dp(6),dp(14),dp(6));
        android.widget.PopupWindow popup=new android.widget.PopupWindow(menu,dp(188),LayoutParams.WRAP_CONTENT,true);
        GradientDrawable bg=new GradientDrawable();bg.setColor(0xfff5f8f5);bg.setCornerRadius(dp(22));
        popup.setBackgroundDrawable(bg);popup.setElevation(dp(12));popup.setOutsideTouchable(true);
        TextView voice=new TextView(c);voice.setText("语音新建");voice.setTextColor(ThemeUi.GREEN);
        voice.setTextSize(17);voice.setTypeface(Typeface.DEFAULT_BOLD);voice.setGravity(Gravity.CENTER_VERTICAL);
        voice.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_voice,0,0,0);
        voice.setCompoundDrawablePadding(dp(16));voice.setPadding(dp(17),0,0,0);
        voice.setOnClickListener(v->{popup.dismiss();((android.app.Activity)c).startActivityForResult(
                new android.content.Intent(c,VoiceActivity.class),710);});
        menu.addView(voice,-1,dp(54));
        for(Tab t:new Tab[]{Tab.DAILY,Tab.WORK,Tab.REPEAT,Tab.TIMER,Tab.NOTES}){
            TextView v=new TextView(c);v.setText(t==Tab.DAILY?"日常待办":t==Tab.WORK?"工作待办":c.getString(t.label));
            v.setTextSize(17);v.setTextColor(ThemeUi.INK);v.setTypeface(Typeface.DEFAULT_BOLD);v.setGravity(Gravity.CENTER_VERTICAL);
            int icon=switch(t){case DAILY->R.drawable.home_daily;case WORK->R.drawable.home_work;default->t.icon;};
            var d=c.getDrawable(icon);d.setBounds(0,0,dp(27),dp(27));v.setCompoundDrawables(d,null,null,null);
            v.setCompoundDrawablePadding(dp(15));v.setPadding(dp(16),0,0,0);
            v.setOnClickListener(x->{popup.dismiss();pick.accept(t);});menu.addView(v,-1,dp(54));
        }
        int[] pos=new int[2];add.getLocationInWindow(pos);add.setRotation(45);
        popup.setOnDismissListener(()->add.setRotation(0));
        popup.showAtLocation(this,Gravity.TOP|Gravity.CENTER_HORIZONTAL,0,Math.max(dp(8),pos[1]-dp(360)));
    }
    private void center(View v,int size) {
        LayoutParams lp=new LayoutParams(dp(size),dp(size),Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        lp.topMargin=dp(BAR_OFFSET+(ROW_HEIGHT-size)/2);
        addView(v,lp);
    }

    int heightWithInset(int bottomInset) {
        return dp(BAR_OFFSET + ROW_HEIGHT + 10) + bottomInset;
    }

    void select(Tab selected) {
        tabs.forEach((tab, item) -> {
            boolean active = tab == selected;
            int tint = active ? ACTIVE : INACTIVE;
            item.target().setSelected(active);
            boolean home=active && tab==Tab.HOME;
            item.icon().setImageResource(home?R.drawable.home_selected:tab.icon);
            item.icon().setImageTintList(home?null:ColorStateList.valueOf(tint));
            item.caption().setTextColor(tint);
            item.caption().setTypeface(Typeface.DEFAULT, active ? Typeface.BOLD : Typeface.NORMAL);
        });
    }

    private void addTab(LinearLayout row, Tab tab, Consumer<Tab> onTab) {
        Context context = getContext();
        LinearLayout target = new LinearLayout(context);
        target.setOrientation(LinearLayout.VERTICAL);
        target.setGravity(Gravity.CENTER);
        target.setContentDescription(context.getText(tab.label));
        target.setFocusable(true);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        target.setBackground(new RippleDrawable(ColorStateList.valueOf(0x28FFFFFF), null, mask));
        target.setOnClickListener(button -> onTab.accept(tab));

        ImageView icon = new ImageView(context);
        icon.setImageResource(tab.icon);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int iconSize = dp(22);
        target.addView(icon, new LinearLayout.LayoutParams(iconSize, iconSize));

        TextView caption = new TextView(context);
        caption.setText(tab.label);
        caption.setTextSize(12);
        caption.setMaxLines(1);
        caption.setGravity(Gravity.CENTER);
        caption.setIncludeFontPadding(false);
        caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams captionParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        captionParams.topMargin = dp(1);
        target.addView(caption, captionParams);

        tabs.put(tab, new TabItem(target, icon, caption));
        row.addView(target, slot());
    }

    private static LinearLayout.LayoutParams slot() {
        return new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1);
    }

    private int dp(int units) {
        return Math.round(units * getResources().getDisplayMetrics().density);
    }
}

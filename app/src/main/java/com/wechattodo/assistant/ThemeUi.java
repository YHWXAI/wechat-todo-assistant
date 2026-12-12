package com.wechattodo.assistant;

import android.app.*;
import android.content.Context;
import android.content.res.ColorStateList;

import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

final class ThemeUi {
    static final int OLIVE=0xffabbb64, GREEN=0xff596727, INK=SoftSurface.INK, RED=0xffb65033;
    static final int MUTED_TEXT = 0xff657169, BUTTON_RADIUS = 16, BUTTON_HEIGHT = 48;
    static int dp(Context c,int n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    // A 36 dp face inside a 48 dp touch target. Keep the visible edge on the page margin.
    static void addBack(LinearLayout header, String description, Runnable action) {
        Context c = header.getContext();
        ImageButton back = new ImageButton(c);
        int inset = dp(c, 6);
        StateListDrawable face = new StateListDrawable();
        face.addState(new int[]{android.R.attr.state_pressed}, new SoftSurface(back, 18, true));
        face.addState(new int[]{}, new SoftSurface(back, 18, false));
        back.setBackground(new InsetDrawable(face, inset));
        back.setStateListAnimator(null);
        back.setPadding(0, 0, 0, 0);
        back.setScaleType(ImageView.ScaleType.CENTER);
        back.setImageResource(R.drawable.ic_back);
        back.setContentDescription(description);
        back.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, 48), dp(c, 48));
        lp.setMarginStart(-inset);
        lp.setMarginEnd(inset);
        header.setClipChildren(false);
        header.setClipToPadding(false);
        header.addView(back, lp);
    }

    static NumberPicker timeWheel(Context context, int maximum, int value, String label, float textPixels) {
        NumberPicker picker = new NumberPicker(context);
        picker.setMinValue(0);
        picker.setMaxValue(maximum);
        boolean twoDigits = maximum < 100;
        if (twoDigits) {
            picker.setFormatter(n -> n < 10 ? "0" + n : Integer.toString(n));
            picker.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        }
        picker.setValue(value);
        picker.setWrapSelectorWheel(twoDigits);
        styleWheel(picker,label,textPixels);
        return picker;
    }

    static void styleWheel(NumberPicker picker, String label, float textPixels) {
        picker.setSelectionDividerHeight(0);
        picker.setTextColor(INK);
        picker.setTextSize(textPixels);
        picker.setContentDescription(label);
    }

    static void buttonSize(TextView v,int size){
        v.setTextSize(size);
        int minimum=dp(v.getContext(),size);
        if(v.getTextSize()<minimum)v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,minimum);
    }

    static final int DISABLED_BG=0xffe1e6e2, DISABLED_INK=0xff747f78;
    static ColorStateList buttonText(int active) {
        return new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},
                new int[]{DISABLED_INK,active});
    }

    static void button(TextView v,boolean primary){
        button(v,primary,BUTTON_RADIUS,BUTTON_HEIGHT);
    }
    static void button(TextView v,boolean primary,int corner,int height){
        Context c=v.getContext();
        StateListDrawable bg=new StateListDrawable();
        GradientDrawable disabled = new GradientDrawable();
        disabled.setCornerRadius(dp(c,corner));
        disabled.setColor(DISABLED_BG);
        bg.addState(new int[]{-android.R.attr.state_enabled}, disabled);
        bg.addState(new int[]{android.R.attr.state_pressed},SoftSurface.button(v,corner,primary,true));
        bg.addState(new int[0],SoftSurface.button(v,corner,primary,false));
        v.setBackgroundTintList(null);
        v.setStateListAnimator(null);
        v.setElevation(0);
        v.setClipToOutline(false);
        v.setBackground(bg);
        v.setTextColor(buttonText(primary?0xff34421d:INK));
        v.setTypeface(Typeface.create(Typeface.DEFAULT,primary?600:500,false));
        buttonSize(v,15);
        v.setLetterSpacing(0);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(c,10),dp(c,6),dp(c,10),dp(c,6));
        v.setMinimumHeight(dp(c,height));
        v.setMinHeight(dp(c,height));
    }

    // Inline icons keep the icon and label centred together at every button width.
    static void buttonIcon(TextView v,int resource){
        String label=v.getText().toString();
        Drawable icon=v.getContext().getDrawable(resource).mutate();
        icon.setTint(v.getCurrentTextColor());
        int size=Math.round(v.getTextSize()*1.4f);
        icon.setBounds(0,0,size,size);
        android.text.SpannableString text=new android.text.SpannableString("\ufffc  "+label);
        text.setSpan(new android.text.style.ImageSpan(icon,android.text.style.DynamicDrawableSpan.ALIGN_CENTER),
                0,1,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        v.setText(text);
        v.setContentDescription(label);
    }

    static TextView emptyMessage(Context context, String message) {
        TextView label = new TextView(context);
        label.setGravity(Gravity.CENTER);
        label.setTextSize(16);
        label.setTextColor(MUTED_TEXT);
        label.setText(message);
        return label;
    }

    static void styleSwitch(Switch toggle) {
        Context c = toggle.getContext();
        toggle.setMinHeight(dp(c,48));
        toggle.setSwitchMinWidth(dp(c,48));
        // Platform tracks can apply alpha even to an opaque tint.
        GradientDrawable track = new GradientDrawable();
        int height = dp(c,16);
        track.setSize(dp(c,34),height);
        track.setCornerRadius(height / 2f);
        track.setColor(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{OLIVE, 0xffd0d8d2}));
        int inset = Math.max(0, (toggle.getThumbDrawable().getIntrinsicHeight() - height) / 2);
        toggle.setTrackTintList(null);
        toggle.setTrackDrawable(new InsetDrawable(track, 0, inset, 0, inset));
        toggle.setThumbTintList(ColorStateList.valueOf(0xffffffff));
    }

    static FrameLayout dialogField(EditText field) {
        Context c = field.getContext();
        field(field);
        FrameLayout holder = new FrameLayout(c);
        holder.setPadding(dp(c,22),dp(c,8),dp(c,22),0);
        holder.addView(field,ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
        return holder;
    }

    static void field(TextView v){
        int p=dp(v.getContext(),14);
        v.setBackgroundTintList(null);
        v.setBackground(SoftSurface.input(v,12));
        v.setMinHeight(dp(v.getContext(),48));
        v.setTextColor(INK);
        v.setHintTextColor(0xff69736e);
        v.setTextSize(16);
        v.setPadding(p,p,p,p);
    }
    static class Builder extends AlertDialog.Builder {
        Builder(Context c){super(c);}
        @Override public Builder setTitle(int id){return setTitle(getContext().getText(id));}
        @Override public Builder setTitle(CharSequence title){
            TextView t=new TextView(getContext());
            int p=dp(getContext(),20);
            t.setGravity(Gravity.CENTER);t.setText(title);t.setTextSize(20);
            t.setTextColor(INK);t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setPadding(p,p,p,p/2);t.setAccessibilityHeading(true);
            setCustomTitle(t);return this;
        }
        @Override public AlertDialog show(){
            AlertDialog d=super.show();style(d);return d;
        }
    }
    static void style(AlertDialog d){
        Context c=d.getContext();
        int gap=dp(c,6);
        for(int id:new int[]{-1,-2,-3}){
            Button b=d.getButton(id);
            if(b==null||b.getVisibility()!=View.VISIBLE)continue;
            boolean danger=b.getText().toString().matches("删除|移除|确认删除|确认清空|放弃");
            button(b,id==-1&&!danger);
            if(danger)b.setTextColor(RED);
            b.setMinWidth(0);b.setMinimumWidth(0);
            if(b.getParent() instanceof LinearLayout bar && bar.getOrientation()==LinearLayout.HORIZONTAL){
                bar.setClipChildren(false);bar.setClipToPadding(false);
                bar.setPadding(2*gap,2*gap,2*gap,2*gap);
                bar.getLayoutParams().height=ViewGroup.LayoutParams.WRAP_CONTENT;
                b.setClipToOutline(false);
                for(int i=0;i<bar.getChildCount();i++)if(!(bar.getChildAt(i) instanceof Button))bar.getChildAt(i).setVisibility(View.GONE);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
                lp.setMargins(gap,0,gap,0);b.setLayoutParams(lp);
            }
        }
        Window w=d.getWindow();
        w.setBackgroundDrawable(new InsetDrawable(c.getDrawable(R.drawable.dialog_surface),dp(c,8)));
        w.setLayout(Math.min(dp(c,354),w.getWindowManager().getCurrentWindowMetrics().getBounds().width()-dp(c,30)),-2);
    }
}

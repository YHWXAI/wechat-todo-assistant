package com.wechattodo.assistant;

import android.app.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** The preview is a draft. Only the primary action commits it. */
public final class SuggestionActivity extends Activity {
    private static final int INK=SoftSurface.INK, MUTED=0xff596c67, GREEN=ThemeUi.GREEN;
    private String id, title;
    private long due;
    private TextView heading, date, clock;
    private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private GradientDrawable surface(int color,int radius){
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(color);bg.setCornerRadius(radius);return bg;
    }
    private LinearLayout box(int direction){
        LinearLayout v=new LinearLayout(this);v.setOrientation(direction);v.setGravity(Gravity.CENTER_VERTICAL);return v;
    }
    private TextView text(String value,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);
        t.setIncludeFontPadding(false);if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);return t;
    }
    private void tap(View v,int color,Runnable action){
        v.setMinimumHeight(dp(48));v.setFocusable(true);
        v.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x18000000),
                surface(color,dp(14)),surface(Color.WHITE,dp(14))));
        v.setOnClickListener(x->action.run());
    }
    private void add(LinearLayout parent,View v,int gap){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(gap);parent.addView(v,lp);
    }
    private Button button(String label,int fg,int bg,Runnable action){
        Button b=new Button(this,null,android.R.attr.borderlessButtonStyle);
        b.setText(label);b.setTextColor(fg);b.setTextSize(16);b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinWidth(0);b.setPadding(dp(6),dp(10),dp(6),dp(10));tap(b,bg,action);ThemeUi.button(b,bg==GREEN);return b;
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        id=getIntent().getData().getLastPathSegment();
        if(!Suggestions.valid(this,id)){finish();return;}
        var p=Suggestions.prefs(this);
        String body=p.getString("body:"+id,"");
        title=state==null?SuggestionPolicy.title(body):state.getString("title",body);
        due=state==null?p.getLong("due:"+id,0):state.getLong("due");
        String pkg=p.getString("pkg:"+id,"");
        var app=MonitoringRules.App.fromPackage(pkg);
        String sender=p.getString("sender:"+id,p.getString("label:"+id,""));
        LinearLayout card=box(LinearLayout.VERTICAL);
        card.setPadding(dp(22),dp(22),dp(22),dp(22));
        TextView caption=text("添加到待办？",20,INK,true);caption.setGravity(Gravity.CENTER);add(card,caption,0);
        card.setClipChildren(false);card.setClipToPadding(false);
        LinearLayout source=box(LinearLayout.HORIZONTAL);
        ImageView icon=new ImageView(this);
        try{icon.setImageDrawable(getPackageManager().getApplicationIcon(pkg));}
        catch(PackageManager.NameNotFoundException e){icon.setImageResource(R.mipmap.ic_launcher);}
        source.setClipChildren(false);icon.setBackground(new SoftSurface(icon,14,false));icon.setPadding(dp(7),dp(7),dp(7),dp(7));source.addView(icon,dp(40),dp(40));
        TextView who=text((app==null?"":app.label+" · ")+sender,14,MUTED,false);
        who.setSingleLine();who.setEllipsize(TextUtils.TruncateAt.END);who.setPadding(dp(9),0,0,0);
        source.addView(who,new LinearLayout.LayoutParams(0,-2,1));add(card,source,18);

        heading=text(title,17,INK,true);heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,R.drawable.ic_suggestion_edit,0);
        heading.setCompoundDrawablePadding(dp(12));tap(heading,Color.TRANSPARENT,this::editTitle);
        add(card,heading,12);
        TextView original=text(p.getString("message:"+id,p.getString("original:"+id,body)),14,MUTED,false);
        original.setLineSpacing(dp(2),1);add(card,original,0);

        LinearLayout time=box(LinearLayout.HORIZONTAL);
        time.setPadding(dp(16),dp(13),dp(16),dp(13));
        ImageView bell=new ImageView(this);bell.setImageResource(R.drawable.ic_reminder);bell.setColorFilter(GREEN);
        time.addView(bell,dp(22),dp(22));
        LinearLayout values=box(LinearLayout.VERTICAL);values.setPadding(dp(12),0,dp(6),0);
        date=text("",13,MUTED,false);clock=text("",21,GREEN,true);
        add(values,date,0);add(values,clock,4);
        time.addView(values,new LinearLayout.LayoutParams(0,-2,1));
        time.addView(text("›",28,GREEN,false));
        tap(time,0xffe4f3ec,this::pick);time.setBackground(new SoftSurface(time,16,true));add(card,time,20);
        LinearLayout actions=box(LinearLayout.HORIZONTAL);actions.setClipChildren(false);
        actions.addView(button("忽略",INK,0xfff0f5f3,()->{Suggestions.finish(this,id);finish();}),
                new LinearLayout.LayoutParams(0,-2,1));
        var lp=new LinearLayout.LayoutParams(0,-2,1);lp.leftMargin=dp(15);
        actions.addView(button("添加待办",Color.WHITE,GREEN,()->{
            if(due<=System.currentTimeMillis()){pick();return;}
            Suggestions.accept(this,id,title,due);finish();
        }),lp);add(card,actions,20);
        ScrollView scroll=new ScrollView(this);scroll.addView(card);
        Dialog dialog=new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);dialog.setContentView(scroll);
        dialog.setOnCancelListener(d->finish());
        Window w=dialog.getWindow();
        w.setBackgroundDrawable(surface(SoftSurface.BG,getResources().getDimensionPixelSize(R.dimen.dialog_corner_radius)));
        w.setTitle("添加待办");w.setDimAmount(.38f);dialog.show();
        w.setLayout(Math.min(dp(380),getWindowManager().getCurrentWindowMetrics().getBounds().width()-dp(36)),-2);
        preview=dialog;
        refresh();
        if(state==null && "edit".equals(getIntent().getAction()))pick();
    }
    private Dialog preview;
    @Override protected void onDestroy(){if(preview!=null)preview.dismiss();super.onDestroy();}
    @Override protected void onSaveInstanceState(Bundle b){
        b.putString("title",title);b.putLong("due",due);super.onSaveInstanceState(b);
    }
    private void refresh(){
        heading.setText(title);heading.setContentDescription("修改待办内容，"+title);
        var t=Instant.ofEpochMilli(due).atZone(ZoneId.systemDefault());
        long days=t.toLocalDate().toEpochDay()-LocalDate.now().toEpochDay();
        String relative=days==0?"今天":days==1?"明天":days==2?"后天":"";
        date.setText(getString(R.string.suggested_day,t.format(DateTimeFormatter.ofPattern(
                t.getYear()==LocalDate.now().getYear()?"M月d日 · E":"yyyy年M月d日 · E",Locale.CHINA))));
        clock.setText(getString(R.string.suggested_clock,relative.isEmpty()?"":relative+"  ",t.format(DateTimeFormatter.ofPattern("HH:mm"))));
    }
    private void pick(){
        var now=ZonedDateTime.now();
        var initial=Instant.ofEpochMilli(due).atZone(now.getZone());
        new DeadlinePickerDialog(this,initial.isAfter(now)?initial:now.plusHours(1),now.toLocalDate()).show(value->{
            if(value<=System.currentTimeMillis()){
                Toast.makeText(this,"请选择未来的提醒时间",Toast.LENGTH_SHORT).show();return;
            }
            due=value;refresh();
        });
    }
    private void editTitle(){
        EditText input=new EditText(this);input.setText(title);input.setSelection(title.length());
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(ManualTaskDialog.MAX_BODY_LENGTH)});
        FrameLayout holder=new FrameLayout(this);holder.setPadding(dp(22),dp(8),dp(22),0);holder.addView(input);
        AlertDialog d=new ThemeUi.Builder(this).setTitle("修改待办内容").setView(holder)
                .setNegativeButton("取消",null).setPositiveButton("确定",null).show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String value=input.getText().toString().strip();
            if(value.isEmpty()){input.setError("请输入待办内容");return;}
            title=value;refresh();d.dismiss();
        });
        input.requestFocus();
    }
}
